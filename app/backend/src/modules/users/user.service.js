const userRepository = require("./user.repository");

const getUsers = async () => {
  return userRepository.findAll();
};

module.exports = { getUsers };
