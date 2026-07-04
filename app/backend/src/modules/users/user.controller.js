const userService = require("./user.service");

const getUsers = async (req, res) => {
  const users = await userService.getUsers();
  res.json({ success: true, data: users });
};

module.exports = { getUsers };
